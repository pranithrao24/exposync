package com.exposync.assessment;

import com.exposync.assessment.AssessmentModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/industry")
@Profile("mysql & !provision-admin")
public class IndustryAssessmentController {
    private final AssessmentOperations assessments;

    public IndustryAssessmentController(AssessmentOperations assessments) {
        this.assessments = assessments;
    }

    @GetMapping("/assessments/candidates")
    ResponseEntity<AssessmentPage<AssessmentCandidate>> listCandidates(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(required = false) @Positive Long sessionId,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(required = false) Boolean eligibleOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.listIndustryCandidates(actor(principal), new AssessmentFilters(
                        search, exposureType, "", sessionId, opportunityId, null, eligibleOnly, page, size)));
    }

    @GetMapping("/sessions/{sessionId}/assessments/candidates")
    ResponseEntity<AssessmentPage<AssessmentCandidate>> listSessionCandidates(
            @PathVariable @Positive long sessionId,
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(required = false) Boolean eligibleOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.listIndustryCandidates(actor(principal), new AssessmentFilters(
                        search, "", "", sessionId, null, null, eligibleOnly, page, size)));
    }

    @GetMapping("/sessions/{sessionId}/mentors")
    ResponseEntity<List<MentorAssignmentView>> listSessionMentors(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.listSessionMentors(actor(principal), sessionId));
    }

    @PostMapping("/sessions/{sessionId}/mentors")
    ResponseEntity<MentorAssignmentView> assignMentor(
            @PathVariable @Positive long sessionId,
            @Valid @RequestBody AssignMentorRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(assessments.assignSessionMentor(actor(principal), sessionId, body.mentorUserId()));
    }

    @DeleteMapping("/sessions/{sessionId}/mentors/{mentorUserId}")
    ResponseEntity<Void> removeMentor(
            @PathVariable @Positive long sessionId,
            @PathVariable @Positive long mentorUserId,
            JwtAuthenticationToken principal) {
        assessments.removeSessionMentor(actor(principal), sessionId, mentorUserId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/assessments")
    ResponseEntity<AssessmentPage<IndustryAssessmentItem>> listAssessments(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(required = false) @Positive Long sessionId,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.listIndustryAssessments(actor(principal), new AssessmentFilters(
                        search, exposureType, status, sessionId, opportunityId, null, null, page, size)));
    }

    @GetMapping("/assessments/{assessmentId}")
    ResponseEntity<IndustryAssessmentDetail> getAssessment(
            @PathVariable @Positive long assessmentId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.getIndustryAssessment(actor(principal), assessmentId));
    }

    @GetMapping("/sessions/{sessionId}/assessments/summary")
    ResponseEntity<SessionAssessmentSummary> getSessionSummary(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.getIndustrySessionSummary(actor(principal), sessionId));
    }

    @PostMapping("/assessments")
    ResponseEntity<IndustryAssessmentDetail> createAssessment(
            @Valid @RequestBody CreateAssessmentRequest body,
            JwtAuthenticationToken principal) {
        IndustryAssessmentDetail created = assessments.createAssessment(
                actor(principal),
                body.bookingParticipantId(),
                body.criterionScores(),
                body.skillRatings(),
                body.mentorFeedback(),
                body.improvementRecommendations(),
                body.internalNotes());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(created);
    }

    @PutMapping("/assessments/{assessmentId}")
    ResponseEntity<IndustryAssessmentDetail> updateDraft(
            @PathVariable @Positive long assessmentId,
            @Valid @RequestBody UpdateAssessmentDraftRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.updateDraftAssessment(
                        actor(principal),
                        assessmentId,
                        body.criterionScores(),
                        body.skillRatings(),
                        body.mentorFeedback(),
                        body.improvementRecommendations(),
                        body.internalNotes()));
    }

    @PostMapping("/assessments/{assessmentId}/submit")
    ResponseEntity<IndustryAssessmentDetail> submitAssessment(
            @PathVariable @Positive long assessmentId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.submitAssessment(actor(principal), assessmentId));
    }

    @PostMapping("/assessments/{assessmentId}/revise")
    ResponseEntity<IndustryAssessmentDetail> reviseAssessment(
            @PathVariable @Positive long assessmentId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(assessments.reviseReturnedAssessment(actor(principal), assessmentId));
    }

    @PostMapping({"/assessments/{assessmentId}/publish", "/assessments/{assessmentId}/finalize"})
    ResponseEntity<IndustryAssessmentDetail> publishAssessment(
            @PathVariable @Positive long assessmentId,
            @Valid @RequestBody(required = false) PublishAssessmentRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(assessments.publishAssessment(
                        actor(principal), assessmentId, body == null ? null : body.reason()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record AssignMentorRequest(@NotNull @Positive Long mentorUserId) {}

    public record CreateAssessmentRequest(
            @NotNull @Positive Long bookingParticipantId,
            List<CriterionInput> criterionScores,
            List<SkillRatingInput> skillRatings,
            @Size(max = 1500) String mentorFeedback,
            @Size(max = 1000) String improvementRecommendations,
            @Size(max = 1000) String internalNotes) {}

    public record UpdateAssessmentDraftRequest(
            List<CriterionInput> criterionScores,
            List<SkillRatingInput> skillRatings,
            @Size(max = 1500) String mentorFeedback,
            @Size(max = 1000) String improvementRecommendations,
            @Size(max = 1000) String internalNotes) {}

    public record PublishAssessmentRequest(@Size(max = 500) String reason) {}
}
