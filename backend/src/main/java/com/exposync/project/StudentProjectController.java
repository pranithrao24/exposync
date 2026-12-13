package com.exposync.project;

import com.exposync.project.ProjectModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Validated
@RequestMapping("/api/v1/student")
@Profile("mysql & !provision-admin")
public class StudentProjectController {
    private final ProjectOperations projects;

    public StudentProjectController(ProjectOperations projects) {
        this.projects = projects;
    }

    @GetMapping("/projects/discover")
    ResponseEntity<ProjectPage<Project>> discoverProjects(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 32) String opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.listStudentAvailableProjects(actor(principal),
                        new ProjectFilters(search, exposureType, "", "", opportunityId, "", page, size)));
    }

    @GetMapping("/projects")
    ResponseEntity<ProjectPage<Project>> listMyProjects(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "") @Size(max = 32) String opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.listStudentProjects(actor(principal),
                        new ProjectFilters(search, exposureType, status, "", opportunityId, "", page, size)));
    }

    @GetMapping("/projects/requests")
    ResponseEntity<ProjectPage<ProjectParticipationRequest>> listMyRequests(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.listStudentParticipationRequests(actor(principal),
                        new ProjectFilters(search, exposureType, status, "", "", "", page, size)));
    }

    @GetMapping("/projects/{projectId}")
    ResponseEntity<Project> getProject(
            @PathVariable @Positive long projectId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.getStudentProject(actor(principal), projectId));
    }

    @PostMapping("/projects/{projectId}/requests")
    ResponseEntity<ProjectParticipationRequest> applyForProject(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody ApplyRequestBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(projects.applyForProject(
                        actor(principal), projectId, body.motivation(), body.preferredTeamName(), body.bookingId()));
    }

    @PostMapping("/projects/requests/{requestId}/withdraw")
    ResponseEntity<ProjectParticipationRequest> withdrawRequest(
            @PathVariable @Positive long requestId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.withdrawParticipationRequest(actor(principal), requestId));
    }

    @PostMapping(value = "/projects/{projectId}/submissions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<ProjectSubmission> submitMultipartDeliverable(
            @PathVariable @Positive long projectId,
            @RequestParam(required = false) @Positive Long milestoneId,
            @RequestParam(required = false) @Size(max = 5000) String textContent,
            @RequestParam(required = false) @Size(max = 500) String repositoryUrl,
            @RequestParam(required = false) @Size(max = 500) String demonstrationUrl,
            @RequestParam(required = false) @Size(max = 1000) String notes,
            @RequestPart(required = false) MultipartFile attachment,
            JwtAuthenticationToken principal) {
        ValidatedAttachment validated = ProjectAttachmentValidator.readOptional(attachment);
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(projects.submitDeliverable(actor(principal), projectId,
                        new ProjectSubmissionSave(
                                milestoneId, textContent, repositoryUrl, demonstrationUrl, notes, validated)));
    }

    @PostMapping(value = "/projects/{projectId}/submissions", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ProjectSubmission> submitJsonDeliverable(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody JsonSubmissionBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(projects.submitDeliverable(actor(principal), projectId,
                        new ProjectSubmissionSave(
                                body.milestoneId(),
                                body.textContent(),
                                body.repositoryUrl(),
                                body.demonstrationUrl(),
                                body.notes(),
                                null)));
    }

    @GetMapping("/projects/{projectId}/submissions/{submissionId}/attachment")
    ResponseEntity<byte[]> downloadAttachment(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long submissionId,
            JwtAuthenticationToken principal) {
        AttachmentDownload download = projects.downloadStudentAttachment(actor(principal), projectId, submissionId);
        return IndustryProjectController.attachmentResponse(download);
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    record ApplyRequestBody(
            @NotBlank @Size(min = 10, max = 1000) String motivation,
            @Size(max = 120) String preferredTeamName,
            @Positive Long bookingId) {}

    record JsonSubmissionBody(
            @Positive Long milestoneId,
            @Size(max = 5000) String textContent,
            @Size(max = 500) String repositoryUrl,
            @Size(max = 500) String demonstrationUrl,
            @Size(max = 1000) String notes) {}
}
