package com.exposync.assessment;

import com.exposync.assessment.AssessmentModels.*;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/student")
@Profile("mysql & !provision-admin")
public class StudentAssessmentController {
    private final AssessmentOperations assessments;

    public StudentAssessmentController(AssessmentOperations assessments) {
        this.assessments = assessments;
    }

    @GetMapping("/assessments")
    ResponseEntity<AssessmentPage<StudentAssessmentResult>> listAssessments(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.listStudentAssessments(actor(principal), new AssessmentFilters(
                        search, exposureType, "", null, null, null, null, page, size)));
    }

    @GetMapping("/assessments/{assessmentId}")
    ResponseEntity<StudentAssessmentResult> getAssessment(
            @PathVariable @Positive long assessmentId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.getStudentAssessment(actor(principal), assessmentId));
    }

    @GetMapping("/skills")
    ResponseEntity<List<StudentVerifiedSkill>> listVerifiedSkills(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.listStudentVerifiedSkills(actor(principal)));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
