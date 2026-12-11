package com.exposync.review;

import com.exposync.opportunity.OpportunityModels.ExposureType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public final class ReviewModels {
    private ReviewModels() {}

    public static final int MAX_REVIEW_COMMENT_LENGTH = 1500;
    public static final int MAX_REVIEW_RESPONSE_LENGTH = 1000;
    public static final int MAX_MODERATION_REASON_LENGTH = 500;

    public enum ReviewModerationStatus {
        PUBLISHED,
        REPORTED,
        HIDDEN,
        REMOVED
    }

    public enum ReviewModerationDecision {
        PUBLISH,
        HIDE,
        REMOVE
    }

    public record EligibleReviewTarget(
            long bookingParticipantId,
            long bookingId,
            String bookingReference,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long sessionId,
            String sessionTitle,
            long industryId,
            String industryName,
            String completedAt,
            Long existingReviewId) {}

    public record ReviewRecord(
            long id,
            long bookingId,
            long bookingParticipantId,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long industryId,
            String industryName,
            Long collegeId,
            String collegeName,
            String departmentName,
            String reviewerDisplayName,
            int rating,
            String comment,
            String createdAt,
            String updatedAt,
            String industryResponse,
            String industryRespondedAt,
            ReviewModerationStatus moderationStatus,
            String moderationReason,
            int reportCount,
            boolean editableByStudent) {}

    public record ReviewRatingSummary(
            BigDecimal averageRating,
            long totalReviews,
            boolean completeAggregate,
            Map<Integer, Long> distribution) {}

    public record ReviewOverviewResponse(
            ReviewPage<ReviewRecord> page,
            ReviewRatingSummary summary) {}

    public record ReviewFilterParams(
            String search,
            String rating,
            String exposureType,
            String moderationStatus,
            Long departmentId,
            Long opportunityId,
            int page,
            int size) {}

    public record ReviewPage<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages) {}
}
