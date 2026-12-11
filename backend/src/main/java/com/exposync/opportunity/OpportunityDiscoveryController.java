package com.exposync.opportunity;

import com.exposync.opportunity.OpportunityModels.DiscoveryFilters;
import com.exposync.opportunity.OpportunityModels.OpportunityDetails;
import com.exposync.opportunity.OpportunityModels.OpportunityPage;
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
@RequestMapping("/api/v1")
@Profile("mysql & !provision-admin")
public class OpportunityDiscoveryController {
    private final OpportunityOperations opportunities;

    public OpportunityDiscoveryController(OpportunityOperations opportunities) {
        this.opportunities = opportunities;
    }

    @GetMapping("/student/opportunities")
    ResponseEntity<OpportunityPage> studentOpportunities(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 120) String location,
            @RequestParam(defaultValue = "") @Size(max = 16) String deliveryMode,
            @RequestParam(defaultValue = "") @Size(max = 16) String pricingType,
            @RequestParam(defaultValue = "") @Size(max = 16) String startDate,
            @RequestParam(defaultValue = "") @Size(max = 16) String endDate,
            @RequestParam(defaultValue = "") @Size(max = 24) String availability,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.listPublishedForStudent(actor(principal),
                        new DiscoveryFilters(search, exposureType, location, deliveryMode, pricingType,
                                startDate, endDate, availability, page, size)));
    }

    @GetMapping("/student/opportunities/{id}")
    ResponseEntity<OpportunityDetails> studentOpportunityDetails(
            @PathVariable @Positive long id,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.getPublishedForStudent(actor(principal), id));
    }

    @GetMapping("/college/opportunities")
    ResponseEntity<OpportunityPage> collegeOpportunities(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 120) String location,
            @RequestParam(defaultValue = "") @Size(max = 16) String deliveryMode,
            @RequestParam(defaultValue = "") @Size(max = 16) String pricingType,
            @RequestParam(defaultValue = "") @Size(max = 16) String startDate,
            @RequestParam(defaultValue = "") @Size(max = 16) String endDate,
            @RequestParam(defaultValue = "") @Size(max = 24) String availability,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.listPublishedForCollege(actor(principal),
                        new DiscoveryFilters(search, exposureType, location, deliveryMode, pricingType,
                                startDate, endDate, availability, page, size)));
    }

    @GetMapping("/college/opportunities/{id}")
    ResponseEntity<OpportunityDetails> collegeOpportunityDetails(
            @PathVariable @Positive long id,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(opportunities.getPublishedForCollege(actor(principal), id));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
