package com.exposync.auth;

import com.exposync.college.CollegeOperations;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth/faculty-invitations")
@Profile("mysql & !provision-admin")
public class FacultyInvitationController {
    private final CollegeOperations college;

    public FacultyInvitationController(CollegeOperations college) {
        this.college = college;
    }

    @PostMapping("/accept")
    ResponseEntity<Void> accept(@Valid @RequestBody Acceptance body, HttpServletRequest request) {
        AuthController.recordAttempt("faculty-invitation:" + request.getRemoteAddr());
        college.acceptInvitation(body.token(), body.password());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    public record Acceptance(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token,
                             @NotBlank @Size(min = 12, max = 72) String password) {}
}
