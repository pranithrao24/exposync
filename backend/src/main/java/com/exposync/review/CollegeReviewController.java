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
@RequestMapping("/api/v1/college/reviews")
@Profile("mysql & !provision-admin")
public class CollegeReviewController {
    private final ReviewOperations reviews;

    public CollegeReviewController(ReviewOperations reviews) {
        this.reviews = reviews;
    }

    @GetMapping
    ResponseEntity<ReviewOverviewResponse> listReviews(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 4) String rating,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String moderationStatus,
            @RequestParam(required = false) @Positive Long departmentId,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviews.listCollegeReviews(actor(principal), new ReviewFilterParams(
                        search, rating, exposureType, moderationStatus, departmentId, opportunityId, page, size)));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
