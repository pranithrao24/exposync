package com.exposync.review;

import com.exposync.review.ReviewModels.*;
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
public class ReviewDiscoveryController {
    private final ReviewOperations reviews;

    public ReviewDiscoveryController(ReviewOperations reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/opportunities/{opportunityId}/reviews")
    ResponseEntity<ReviewOverviewResponse> listOpportunityReviews(
            @PathVariable @Positive long opportunityId,
            @RequestParam(defaultValue = "") @Size(max = 4) String rating,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviews.listOpportunityDiscoveryReviews(actor(principal), opportunityId, rating, page, size));
    }

    @GetMapping("/industries/{industryId}/rating-summary")
    ResponseEntity<ReviewRatingSummary> industryRatingSummary(
            @PathVariable @Positive long industryId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviews.getIndustryRatingSummary(actor(principal), industryId));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
