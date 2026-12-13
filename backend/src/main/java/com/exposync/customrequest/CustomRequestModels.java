package com.exposync.customrequest;

import com.exposync.opportunity.OpportunityModels.DeliveryMode;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;

import java.math.BigDecimal;
import java.util.List;

public final class CustomRequestModels {
    private CustomRequestModels() {}

    public enum CustomRequestStatus {
        DRAFT,
        SUBMITTED,
        UNDER_REVIEW,
        APPROVED,
        REJECTED,
        SCHEDULED,
        WITHDRAWN,
        CANCELLED
    }

    public enum CustomRequestDecisionAction {
        UNDER_REVIEW,
        APPROVE,
        REJECT
    }

    public enum CollegeScheduleResponseAction {
        ACCEPT,
        DECLINE
    }

    public record IndustryOption(long id, String name) {}

    public record CustomRequestHistoryEntry(
            long id,
            long actorId,
            String actorName,
            String fromStatus,
            String toStatus,
            String eventType,
            String remarks,
            String occurredAt) {}

    public record CustomExposureRequest(
            long id,
            long collegeId,
            String collegeName,
            long industryId,
            String industryName,
            String requestedByName,
            String title,
            ExposureType exposureType,
            String description,
            Long departmentId,
            String departmentName,
            int participantCount,
            String preferredStartDate,
            String preferredEndDate,
            String learningObjectives,
            String specialRequirements,
            String additionalNotes,
            CustomRequestStatus status,
            String reviewerRemarks,
            String reviewedByName,
            String reviewedAt,
            String proposedStartAt,
            String proposedEndAt,
            DeliveryMode proposedDeliveryMode,
            String proposedLocation,
            Integer proposedCapacity,
            PricingType proposedPricingType,
            BigDecimal proposedPrice,
            String proposedCurrency,
            String scheduleProposalNotes,
            String collegeScheduleResponse,
            String collegeScheduleRemarks,
            String collegeScheduleRespondedAt,
            Long resultingOpportunityId,
            Long resultingSessionId,
            String scheduledAt,
            List<CustomRequestHistoryEntry> history,
            String createdAt,
            String updatedAt) {}

    public record CustomRequestPage(
            List<CustomExposureRequest> items,
            long total,
            int page,
            int size) {}

    public record CustomRequestFilters(
            String search,
            String exposureType,
            String status,
            String industryId,
            String collegeId,
            int page,
            int size) {}

    public record CustomRequestSave(
            Long industryId,
            String title,
            ExposureType exposureType,
            String description,
            Long departmentId,
            String departmentName,
            Integer participantCount,
            String preferredStartDate,
            String preferredEndDate,
            String learningObjectives,
            String specialRequirements,
            String additionalNotes,
            Boolean submitImmediately) {}

    public record ScheduleProposalSave(
            String startAt,
            String endAt,
            DeliveryMode deliveryMode,
            String location,
            Integer capacity,
            PricingType pricingType,
            BigDecimal price,
            String currency,
            String notes) {}

    public record ScheduleConfirmSave(
            Long opportunityId,
            String opportunityTitle,
            String sessionTitle,
            String startAt,
            String endAt,
            DeliveryMode deliveryMode,
            String location,
            Integer capacity,
            PricingType pricingType,
            BigDecimal price,
            String currency,
            String eligibilityCriteria,
            String safetyNotes) {}
}
