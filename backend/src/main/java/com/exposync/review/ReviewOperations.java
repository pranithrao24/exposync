package com.exposync.review;

import com.exposync.review.ReviewModels.*;

import java.util.List;

public interface ReviewOperations {
    List<EligibleReviewTarget> listEligibleReviewTargets(long actorId);

    ReviewOverviewResponse listStudentReviews(long actorId, ReviewFilterParams filters);

    ReviewRecord submitReview(long actorId, long bookingId, Long bookingParticipantId, int rating, String comment);

    ReviewRecord updateReview(long actorId, long reviewId, int rating, String comment);

    ReviewOverviewResponse listCollegeReviews(long actorId, ReviewFilterParams filters);

    ReviewOverviewResponse listIndustryReviews(long actorId, ReviewFilterParams filters);

    ReviewRecord respondToIndustryReview(long actorId, long reviewId, String responseText);

    ReviewRecord reportReview(long actorId, long reviewId, String reason);

    ReviewOverviewResponse listAdminReviews(ReviewFilterParams filters);

    ReviewRecord moderateReview(long actorId, long reviewId, ReviewModerationDecision decision, String reason);

    ReviewOverviewResponse listOpportunityDiscoveryReviews(long actorId, long opportunityId, String ratingFilter, int page, int size);

    ReviewRatingSummary getIndustryRatingSummary(long actorId, long industryId);
}
