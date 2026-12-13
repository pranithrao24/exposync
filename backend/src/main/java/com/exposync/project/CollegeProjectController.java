package com.exposync.project;

import com.exposync.project.ProjectModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

@RestController
@Validated
@RequestMapping("/api/v1/college")
@Profile("mysql & !provision-admin")
public class CollegeProjectController {
    private final ProjectOperations projects;

    public CollegeProjectController(ProjectOperations projects) {
        this.projects = projects;
    }

    @GetMapping("/projects")
    ResponseEntity<ProjectPage<CollegeProjectMonitorRecord>> listMonitoring(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "") @Size(max = 32) String departmentId,
            @RequestParam(defaultValue = "") @Size(max = 32) String opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.listCollegeProjectMonitoring(actor(principal),
                        new ProjectFilters(search, exposureType, status, departmentId, opportunityId, "", page, size)));
    }

    @GetMapping("/projects/available")
    ResponseEntity<ProjectPage<Project>> listAvailableProjects(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 32) String opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.listCollegeAvailableProjects(actor(principal),
                        new ProjectFilters(search, exposureType, "", "", opportunityId, "", page, size)));
    }

    @GetMapping("/projects/requests")
    ResponseEntity<ProjectPage<ProjectParticipationRequest>> listRequests(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.listCollegeParticipationRequests(actor(principal),
                        new ProjectFilters(search, exposureType, status, "", "", "", page, size)));
    }

    @GetMapping("/projects/{projectId}")
    ResponseEntity<Project> getProject(
            @PathVariable @Positive long projectId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.getCollegeProject(actor(principal), projectId));
    }

    @PostMapping("/projects/requests/{requestId}/decision")
    ResponseEntity<ProjectParticipationRequest> reviewRequest(
            @PathVariable @Positive long requestId,
            @Valid @RequestBody RequestDecisionBody body,
            JwtAuthenticationToken principal) {
        ProjectParticipationStatus resolved = switch (body.decision().strip().toUpperCase(Locale.ROOT)) {
            case "APPROVE", "APPROVED" -> ProjectParticipationStatus.APPROVED;
            case "NOMINATE", "NOMINATED" -> ProjectParticipationStatus.NOMINATED;
            case "REJECT", "REJECTED" -> ProjectParticipationStatus.REJECTED;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Decision must be NOMINATE, APPROVE or REJECT.");
        };
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.reviewCollegeParticipationRequest(
                        actor(principal), requestId, resolved, body.remarks(), body.teamName()));
    }

    @PostMapping("/projects/{projectId}/nominations")
    ResponseEntity<ProjectParticipationRequest> nominateStudent(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody NominationBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(projects.nominateStudent(
                        actor(principal), projectId, body.studentUserId(),
                        body.bookingId(), body.teamName(), body.remarks()));
    }

    @GetMapping("/projects/{projectId}/submissions/{submissionId}/attachment")
    ResponseEntity<byte[]> downloadAttachment(
            @PathVariable @Positive long projectId,
            @PathVariable @Positive long submissionId,
            JwtAuthenticationToken principal) {
        AttachmentDownload download = projects.downloadCollegeAttachment(actor(principal), projectId, submissionId);
        return IndustryProjectController.attachmentResponse(download);
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    record RequestDecisionBody(
            @NotBlank @Size(max = 24) String decision,
            @Size(max = 500) String remarks,
            @Size(max = 120) String teamName) {}

    record NominationBody(
            @NotNull @Positive Long studentUserId,
            @Positive Long bookingId,
            @Size(max = 120) String teamName,
            @Size(max = 500) String remarks) {}
}
