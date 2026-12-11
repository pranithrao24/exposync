package com.exposync.opportunity;

import com.exposync.opportunity.OpportunityModels.*;
import jakarta.validation.Valid;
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
import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/industry")
@Profile("mysql & !provision-admin")
public class IndustryOpportunityController {
    private final OpportunityOperations opportunities;

    public IndustryOpportunityController(OpportunityOperations opportunities) {
        this.opportunities = opportunities;
    }

    @GetMapping("/opportunities")
    ResponseEntity<OpportunityPage> listOpportunities(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 16) String status,
            @RequestParam(defaultValue = "") @Size(max = 16) String pricingType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.listIndustryOpportunities(actor(principal),
                        new IndustryFilters(search, exposureType, status, pricingType, page, size)));
    }

    @GetMapping("/opportunities/{id}")
    ResponseEntity<Opportunity> getOpportunity(@PathVariable @Positive long id, JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.getIndustryOpportunity(actor(principal), id));
    }

    @PostMapping("/opportunities")
    ResponseEntity<Opportunity> createOpportunity(@Valid @RequestBody OpportunityRequest body,
                                                  JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(opportunities.createOpportunity(actor(principal), toSave(body)));
    }

    @PutMapping("/opportunities/{id}")
    ResponseEntity<Opportunity> updateOpportunity(@PathVariable @Positive long id,
                                                  @Valid @RequestBody OpportunityRequest body,
                                                  JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.updateOpportunity(actor(principal), id, toSave(body)));
    }

    @PatchMapping("/opportunities/{id}/status")
    ResponseEntity<Opportunity> updateOpportunityStatus(@PathVariable @Positive long id,
                                                        @Valid @RequestBody OpportunityStatusRequest body,
                                                        JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.updateOpportunityStatus(actor(principal), id, body.status()));
    }

    @GetMapping("/sessions")
    ResponseEntity<List<OpportunitySession>> listSessions(
            @RequestParam(required = false) @Positive Long opportunityId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.listIndustrySessions(actor(principal), opportunityId));
    }

    @GetMapping("/opportunities/{opportunityId}/sessions")
    ResponseEntity<List<OpportunitySession>> listOpportunitySessions(
            @PathVariable @Positive long opportunityId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.listIndustrySessions(actor(principal), opportunityId));
    }

    @PostMapping("/opportunities/{opportunityId}/sessions")
    ResponseEntity<OpportunitySession> createSession(
            @PathVariable @Positive long opportunityId,
            @Valid @RequestBody SessionRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(opportunities.createSession(actor(principal), opportunityId, toSessionSave(body)));
    }

    @PutMapping("/opportunities/{opportunityId}/sessions/{sessionId}")
    ResponseEntity<OpportunitySession> updateSession(
            @PathVariable @Positive long opportunityId,
            @PathVariable @Positive long sessionId,
            @Valid @RequestBody SessionRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.updateSession(actor(principal), opportunityId, sessionId, toSessionSave(body)));
    }

    @PatchMapping("/opportunities/{opportunityId}/sessions/{sessionId}/status")
    ResponseEntity<OpportunitySession> updateSessionStatus(
            @PathVariable @Positive long opportunityId,
            @PathVariable @Positive long sessionId,
            @Valid @RequestBody SessionStatusRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.updateSessionStatus(actor(principal), opportunityId, sessionId, body.state()));
    }

    private static OpportunitySave toSave(OpportunityRequest body) {
        return new OpportunitySave(
                body.title(), body.exposureType(), body.description(), body.deliveryMode(),
                body.location(), body.pricingType(), body.basePrice(), body.currency(),
                body.eligibilityCriteria(), body.safetyNotes(), body.status());
    }

    private static SessionSave toSessionSave(SessionRequest body) {
        return new SessionSave(
                body.title(), body.startAt(), body.endAt(), body.capacity(),
                body.pricingType(), body.price(), body.currency(), body.state());
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record OpportunityRequest(
            @Size(max = 160) String title,
            @NotNull ExposureType exposureType,
            @Size(max = 2000) String description,
            @NotNull DeliveryMode deliveryMode,
            @Size(max = 255) String location,
            @NotNull PricingType pricingType,
            BigDecimal basePrice,
            @Size(max = 3) String currency,
            @Size(max = 500) String eligibilityCriteria,
            @Size(max = 1000) String safetyNotes,
            OpportunityStatus status) {}

    public record OpportunityStatusRequest(@NotNull OpportunityStatus status) {}

    public record SessionRequest(
            @Size(max = 120) String title,
            String startAt,
            String endAt,
            int capacity,
            @NotNull PricingType pricingType,
            BigDecimal price,
            @Size(max = 3) String currency,
            SessionState state) {}

    public record SessionStatusRequest(@NotNull SessionState state) {}
}
