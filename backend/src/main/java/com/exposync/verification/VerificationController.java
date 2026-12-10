package com.exposync.verification;

import com.exposync.college.CollegeOperations;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/verification")
@Profile("mysql & !provision-admin")
public class VerificationController {
    private final CollegeOperations college;

    public VerificationController(CollegeOperations college) {
        this.college = college;
    }

    @GetMapping("/students")
    List<Pending> students(JwtAuthenticationToken principal) {
        return college.students(actor(principal), "", "PENDING", null, 0, 100).items().stream()
                .map(student -> new Pending(student.id(), student.name(), "STUDENT", student.email())).toList();
    }

    @PostMapping("/students/{id}/approve")
    public ResponseEntity<Void> approveStudent(@PathVariable long id, @Valid @RequestBody Confirmation confirmation,
                                               JwtAuthenticationToken principal) {
        college.approveStudent(actor(principal), id, confirmation.identityAndEmailVerified());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/students/{id}/reject")
    ResponseEntity<Void> rejectStudent(@PathVariable long id, @Valid @RequestBody Rejection rejection,
                                       JwtAuthenticationToken principal) {
        college.rejectStudent(actor(principal), id, rejection.reason());
        return ResponseEntity.noContent().build();
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record Pending(long id, String name, String kind, String email) {}
    public record Confirmation(boolean identityAndEmailVerified) {}
    public record Rejection(@NotBlank @Size(max = 500) String reason) {}
}
