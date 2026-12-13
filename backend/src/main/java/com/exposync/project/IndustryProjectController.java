package com.exposync.project;

import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.project.ProjectModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/industry")
@Profile("mysql & !provision-admin")
public class IndustryProjectController {
    private final ProjectOperations projects;

    public IndustryProjectController(ProjectOperations projects) {
        this.projects = projects;
    }

    @GetMapping("/projects")
    ResponseEntity<ProjectPage<Project>> listProjects(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "") @Size(max = 32) String opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.listIndustryProjects(actor(principal),
                        new ProjectFilters(search, exposureType, status, "", opportunityId, "", page, size)));
    }

    @GetMapping("/projects/{projectId}")
    ResponseEntity<Project> getProject(
            @PathVariable @Positive long projectId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.getIndustryProject(actor(principal), projectId));
    }

    @PostMapping("/projects")
    ResponseEntity<Project> createProject(
            @Valid @RequestBody ProjectRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(projects.createProject(actor(principal), toSave(body)));
    }

    @PutMapping("/projects/{projectId}")
    ResponseEntity<Project> updateProject(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody ProjectRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.updateProject(actor(principal), projectId, toSave(body)));
    }

    @PostMapping("/projects/{projectId}/publish")
    ResponseEntity<Project> publishProject(
            @PathVariable @Positive long projectId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.publishProject(actor(principal), projectId));
    }

    @PostMapping("/projects/{projectId}/mentor")
    ResponseEntity<Project> assignMentor(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody MentorRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.assignMentor(actor(principal), projectId, body.mentorUserId()));
    }

    @PostMapping("/projects/{projectId}/milestones")
    ResponseEntity<ProjectMilestone> addMilestone(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody MilestoneRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(projects.addMilestone(actor(principal), projectId,
                        new MilestoneSave(body.title(), body.description(), body.dueDate(), body.sequenceNo())));
    }

    @PostMapping("/projects/{projectId}/participants")
    ResponseEntity<Project> assignParticipant(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody ParticipantRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(projects.assignParticipant(
                        actor(principal), projectId, body.studentUserId(), body.bookingId(), body.teamName()));
    }

    @DeleteMapping("/projects/{projectId}/participants/{studentUserId}")
    ResponseEntity<Project> removeParticipant(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long studentUserId,
            @RequestParam(defaultValue = "Removed by industry manager.") @Size(max = 200) String reason,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.removeParticipant(actor(principal), projectId, studentUserId, reason));
    }

    @PostMapping("/projects/{projectId}/submissions/{submissionId}/review")
    ResponseEntity<ProjectSubmission> reviewSubmission(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long submissionId,
            @Valid @RequestBody ReviewRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.reviewSubmission(
                        actor(principal), projectId, submissionId, body.decision(), body.feedback()));
    }

    @GetMapping("/projects/{projectId}/submissions/{submissionId}/attachment")
    ResponseEntity<byte[]> downloadAttachment(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long submissionId,
            JwtAuthenticationToken principal) {
        AttachmentDownload download = projects.downloadIndustryAttachment(actor(principal), projectId, submissionId);
        return attachmentResponse(download);
    }

    @PostMapping("/projects/{projectId}/complete")
    ResponseEntity<Project> completeProject(
            @PathVariable @Positive long projectId,
            @RequestBody(required = false) @Valid LifecycleReasonRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.completeProject(actor(principal), projectId, body == null ? null : body.reason()));
    }

    @PostMapping("/projects/{projectId}/close")
    ResponseEntity<Project> closeProject(
            @PathVariable @Positive long projectId,
            @RequestBody(required = false) @Valid LifecycleReasonRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.closeProject(actor(principal), projectId, body == null ? null : body.reason()));
    }

    @PostMapping("/projects/{projectId}/cancel")
    ResponseEntity<Project> cancelProject(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody LifecycleReasonRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.cancelProject(actor(principal), projectId, body.reason()));
    }

    static ResponseEntity<byte[]> attachmentResponse(AttachmentDownload download) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(download.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + download.fileName().replace("\"", "") + "\"")
                .header("X-Content-Type-Options", "nosniff")
                .body(download.content());
    }

    private static ProjectSave toSave(ProjectRequest body) {
        List<MilestoneSave> milestones = body.milestones() == null ? List.of() : body.milestones().stream()
                .map(m -> new MilestoneSave(m.title(), m.description(), m.dueDate(), m.sequenceNo()))
                .toList();
        return new ProjectSave(
                body.title(),
                body.description(),
                body.opportunityId(),
                body.exposureType(),
                body.mode(),
                body.teamName(),
                body.mentorUserId(),
                body.objectives(),
                body.requirements(),
                body.submissionInstructions(),
                body.capacity(),
                body.startDate(),
                body.deadline(),
                body.publish(),
                milestones);
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    record MilestoneRequest(
            @NotBlank @Size(min = 3, max = 160) String title,
            @Size(max = 1000) String description,
            @Size(max = 24) String dueDate,
            Integer sequenceNo) {}

    record ProjectRequest(
            @NotBlank @Size(min = 3, max = 160) String title,
            @NotBlank @Size(min = 10, max = 2000) String description,
            @Positive Long opportunityId,
            ExposureType exposureType,
            ProjectMode mode,
            @Size(max = 120) String teamName,
            @Positive Long mentorUserId,
            @NotBlank @Size(min = 10, max = 1500) String objectives,
            @Size(max = 1500) String requirements,
            @Size(max = 1000) String submissionInstructions,
            Integer capacity,
            @NotBlank @Size(max = 24) String startDate,
            @NotBlank @Size(max = 24) String deadline,
            Boolean publish,
            @Valid List<MilestoneRequest> milestones) {}

    record MentorRequest(@NotNull @Positive Long mentorUserId) {}

    record ParticipantRequest(
            @NotNull @Positive Long studentUserId,
            @Positive Long bookingId,
            @Size(max = 120) String teamName) {}

    record ReviewRequest(
            @NotNull SubmissionDecision decision,
            @NotBlank @Size(min = 3, max = 2000) String feedback) {}

    record LifecycleReasonRequest(@Size(max = 500) String reason) {}
}
