package com.exposync.assessment;

import com.exposync.assessment.AssessmentModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/college")
@Profile("mysql & !provision-admin")
public class CollegeAssessmentController {
    private final AssessmentOperations assessments;

    public CollegeAssessmentController(AssessmentOperations assessments) {
        this.assessments = assessments;
    }

    @GetMapping("/assessments")
    ResponseEntity<CollegeAssessmentResponse> listAssessments(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(required = false) @Positive Long departmentId,
            @RequestParam(required = false) @Positive Long sessionId,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.listCollegeAssessments(actor(principal), new AssessmentFilters(
                        search, exposureType, status, sessionId, opportunityId, departmentId, null, page, size)));
    }

    @GetMapping("/assessments/{assessmentId}")
    ResponseEntity<CollegeAssessmentRecord> getAssessment(
            @PathVariable @Positive long assessmentId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.getCollegeAssessment(actor(principal), assessmentId));
    }

    @GetMapping("/bookings/{bookingId}/assessments")
    ResponseEntity<CollegeAssessmentResponse> listBookingAssessments(
            @PathVariable @Positive long bookingId,
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.listCollegeBookingAssessments(actor(principal), bookingId, new AssessmentFilters(
                        search, "", status, null, null, null, null, page, size)));
    }

    @GetMapping("/sessions/{sessionId}/assessments/summary")
    ResponseEntity<SessionAssessmentSummary> getSessionSummary(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.getCollegeSessionSummary(actor(principal), sessionId));
    }

    @PostMapping("/assessments/{assessmentId}/review")
    ResponseEntity<CollegeAssessmentRecord> reviewAssessment(
            @PathVariable @Positive long assessmentId,
            @Valid @RequestBody CollegeReviewRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.reviewAssessment(
                        actor(principal), assessmentId, body.decision(), body.rationale()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record CollegeReviewRequest(
            @NotNull AssessmentReviewDecision decision,
            @NotBlank @Size(min = 5, max = 1000) String rationale) {}
}
