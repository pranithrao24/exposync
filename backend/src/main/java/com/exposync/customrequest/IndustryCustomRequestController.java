package com.exposync.customrequest;

import com.exposync.customrequest.CustomRequestModels.*;
import com.exposync.opportunity.OpportunityModels.DeliveryMode;
import com.exposync.opportunity.OpportunityModels.PricingType;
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

import java.math.BigDecimal;

@RestController
@Validated
@RequestMapping("/api/v1/industry")
@Profile("mysql & !provision-admin")
public class IndustryCustomRequestController {
    private final CustomRequestOperations customRequests;

    public IndustryCustomRequestController(CustomRequestOperations customRequests) {
        this.customRequests = customRequests;
    }

    @GetMapping("/custom-requests")
    ResponseEntity<CustomRequestPage> listIncoming(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "") @Size(max = 32) String collegeId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.listIndustryRequests(actor(principal),
                        new CustomRequestFilters(search, exposureType, status, "", collegeId, page, size)));
    }

    @GetMapping("/custom-requests/{requestId}")
    ResponseEntity<CustomExposureRequest> getRequest(
            @PathVariable @Positive long requestId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.getIndustryRequest(actor(principal), requestId));
    }

    @PostMapping("/custom-requests/{requestId}/decision")
    ResponseEntity<CustomExposureRequest> decide(
            @PathVariable @Positive long requestId,
            @Valid @RequestBody DecisionBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.decideIndustryRequest(
                        actor(principal), requestId, body.action(), body.remarks()));
    }

    @PostMapping("/custom-requests/{requestId}/propose-schedule")
    ResponseEntity<CustomExposureRequest> proposeSchedule(
            @PathVariable @Positive long requestId,
            @Valid @RequestBody ScheduleProposalBody body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.proposeSchedule(
                        actor(principal), requestId,
                        new ScheduleProposalSave(
                                body.startAt(), body.endAt(), body.deliveryMode(), body.location(),
                                body.capacity(), body.pricingType(), body.price(), body.currency(), body.notes())));
    }

    @PostMapping("/custom-requests/{requestId}/schedule")
    ResponseEntity<CustomExposureRequest> schedule(
            @PathVariable @Positive long requestId,
            @RequestBody(required = false) @Valid ScheduleConfirmBody body,
            JwtAuthenticationToken principal) {
        ScheduleConfirmSave save = body == null ? null : new ScheduleConfirmSave(
                body.opportunityId(), body.opportunityTitle(), body.sessionTitle(),
                body.startAt(), body.endAt(), body.deliveryMode(), body.location(),
                body.capacity(), body.pricingType(), body.price(), body.currency(),
                body.eligibilityCriteria(), body.safetyNotes());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.scheduleApprovedRequest(actor(principal), requestId, save));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    record DecisionBody(
            @NotNull CustomRequestDecisionAction action,
            @Size(max = 500) String remarks) {}

    record ScheduleProposalBody(
            @NotBlank @Size(max = 40) String startAt,
            @NotBlank @Size(max = 40) String endAt,
            @NotNull DeliveryMode deliveryMode,
            @Size(max = 255) String location,
            Integer capacity,
            PricingType pricingType,
            BigDecimal price,
            @Size(max = 3) String currency,
            @Size(max = 500) String notes) {}

    record ScheduleConfirmBody(
            @Positive Long opportunityId,
            @Size(max = 160) String opportunityTitle,
            @Size(max = 120) String sessionTitle,
            @Size(max = 40) String startAt,
            @Size(max = 40) String endAt,
            DeliveryMode deliveryMode,
            @Size(max = 255) String location,
            Integer capacity,
            PricingType pricingType,
            BigDecimal price,
            @Size(max = 3) String currency,
            @Size(max = 500) String eligibilityCriteria,
            @Size(max = 1000) String safetyNotes) {}
}
