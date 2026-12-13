package com.exposync.customrequest;

import com.exposync.customrequest.CustomRequestModels.*;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/college")
@Profile("mysql & !provision-admin")
public class CollegeCustomRequestController {
    private final CustomRequestOperations customRequests;

    public CollegeCustomRequestController(CustomRequestOperations customRequests) {
        this.customRequests = customRequests;
    }

    @GetMapping("/industries")
    ResponseEntity<List<IndustryOption>> verifiedIndustries(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.listVerifiedIndustries(actor(principal)));
    }

    @GetMapping("/custom-requests")
    ResponseEntity<CustomRequestPage> listRequests(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "") @Size(max = 32) String industryId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.listCollegeRequests(actor(principal),
                        new CustomRequestFilters(search, exposureType, status, industryId, "", page, size)));
    }

    @GetMapping("/custom-requests/{requestId}")
    ResponseEntity<CustomExposureRequest> getRequest(
            @PathVariable @Positive long requestId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.getCollegeRequest(actor(principal), requestId));
    }

    @PostMapping("/custom-requests")
    ResponseEntity<CustomExposureRequest> createRequest(
            @Valid @RequestBody CollegeRequestBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(customRequests.createCollegeRequest(actor(principal), toSave(body)));
    }

    @PutMapping("/custom-requests/{requestId}")
    ResponseEntity<CustomExposureRequest> updateDraft(
            @PathVariable @Positive long requestId,
            @Valid @RequestBody CollegeRequestBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.updateCollegeRequest(actor(principal), requestId, toSave(body)));
    }

    @PostMapping("/custom-requests/{requestId}/submit")
    ResponseEntity<CustomExposureRequest> submitDraft(
            @PathVariable @Positive long requestId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.submitCollegeRequest(actor(principal), requestId));
    }

    @PostMapping("/custom-requests/{requestId}/respond-schedule")
    ResponseEntity<CustomExposureRequest> respondToSchedule(
            @PathVariable @Positive long requestId,
            @Valid @RequestBody ScheduleResponseBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.respondToScheduleProposal(
                        actor(principal), requestId, body.decision(), body.remarks()));
    }

    @PostMapping("/custom-requests/{requestId}/cancel")
    ResponseEntity<CustomExposureRequest> cancelRequest(
            @PathVariable @Positive long requestId,
            @RequestBody(required = false) @Valid ReasonBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.cancelCollegeRequest(
                        actor(principal), requestId, body == null ? null : body.reason(), false));
    }

    @PostMapping("/custom-requests/{requestId}/withdraw")
    ResponseEntity<CustomExposureRequest> withdrawRequest(
            @PathVariable @Positive long requestId,
            @RequestBody(required = false) @Valid ReasonBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.cancelCollegeRequest(
                        actor(principal), requestId, body == null ? null : body.reason(), true));
    }

    private static CustomRequestSave toSave(CollegeRequestBody body) {
        return new CustomRequestSave(
                body.industryId(),
                body.title(),
                body.exposureType(),
                body.description(),
                body.departmentId(),
                body.departmentName(),
                body.participantCount(),
                body.preferredStartDate(),
                body.preferredEndDate(),
                body.learningObjectives(),
                body.specialRequirements(),
                body.additionalNotes(),
                body.submitImmediately());
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    record CollegeRequestBody(
            @NotNull @Positive Long industryId,
            @NotBlank @Size(min = 3, max = 160) String title,
            @NotNull ExposureType exposureType,
            @Size(max = 2000) String description,
            @Positive Long departmentId,
            @Size(max = 120) String departmentName,
            @NotNull @Min(1) @Max(500) Integer participantCount,
            @NotBlank @Size(max = 24) String preferredStartDate,
            @NotBlank @Size(max = 24) String preferredEndDate,
            @NotBlank @Size(min = 10, max = 1500) String learningObjectives,
            @Size(max = 1000) String specialRequirements,
            @Size(max = 1000) String additionalNotes,
            Boolean submitImmediately) {}

    record ScheduleResponseBody(
            @NotNull CollegeScheduleResponseAction decision,
            @Size(max = 500) String remarks) {}

    record ReasonBody(@Size(max = 500) String reason) {}
}
