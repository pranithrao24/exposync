package com.exposync.review;

import com.exposync.review.ReviewModels.*;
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

@RestController
@Validated
@RequestMapping("/api/v1/admin/reviews")
@Profile("mysql & !provision-admin")
public class AdminReviewController {
    private final ReviewOperations reviews;

    public AdminReviewController(ReviewOperations reviews) {
        this.reviews = reviews;
    }

    @GetMapping
    ResponseEntity<ReviewOverviewResponse> listReviews(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 4) String rating,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String moderationStatus,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviews.listAdminReviews(new ReviewFilterParams(
                        search, rating, exposureType, moderationStatus, null, opportunityId, page, size)));
    }

    @PostMapping("/{reviewId}/moderate")
    ResponseEntity<ReviewRecord> moderate(
            @PathVariable @Positive long reviewId,
            @Valid @RequestBody ModerateReviewRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviews.moderateReview(actor(principal), reviewId, body.decision(), body.reason()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record ModerateReviewRequest(
            @NotNull ReviewModerationDecision decision,
            @NotBlank @Size(min = 5, max = 500) String reason) {}
}
