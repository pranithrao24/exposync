package com.exposync.review;

import com.exposync.review.ReviewModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/student/reviews")
@Profile("mysql & !provision-admin")
public class StudentReviewController {
    private final ReviewOperations reviews;

    public StudentReviewController(ReviewOperations reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/eligible")
    ResponseEntity<List<EligibleReviewTarget>> listEligible(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviews.listEligibleReviewTargets(actor(principal)));
    }

    @GetMapping
    ResponseEntity<ReviewOverviewResponse> listReviews(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 4) String rating,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String moderationStatus,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviews.listStudentReviews(actor(principal), new ReviewFilterParams(
                        search, rating, exposureType, moderationStatus, null, opportunityId, page, size)));
    }

    @PostMapping
    ResponseEntity<ReviewRecord> submitReview(
            @Valid @RequestBody SubmitReviewRequest body,
            JwtAuthenticationToken principal) {
        ReviewRecord created = reviews.submitReview(
                actor(principal), body.bookingId(), body.bookingParticipantId(), body.rating(), body.comment());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(created);
    }

    @PutMapping("/{reviewId}")
    ResponseEntity<ReviewRecord> updateReview(
            @PathVariable @Positive long reviewId,
            @Valid @RequestBody UpdateReviewRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviews.updateReview(actor(principal), reviewId, body.rating(), body.comment()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record SubmitReviewRequest(
            @NotNull @Positive Long bookingId,
            @Positive Long bookingParticipantId,
            @NotNull @Min(1) @Max(5) Integer rating,
            @NotBlank @Size(min = 10, max = 1500) String comment) {}

    public record UpdateReviewRequest(
            @NotNull @Min(1) @Max(5) Integer rating,
            @NotBlank @Size(min = 10, max = 1500) String comment) {}
}
