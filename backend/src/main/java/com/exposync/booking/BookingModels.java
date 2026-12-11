package com.exposync.booking;

import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;

import java.math.BigDecimal;
import java.util.List;

public final class BookingModels {
    private BookingModels() {}

    public enum ParticipationStatus {
        SUBMITTED, UNDER_REVIEW, NOMINATED, APPROVED, REJECTED, WITHDRAWN
    }

    public enum ParticipationDecisionAction {
        UNDER_REVIEW, NOMINATE, APPROVE, REJECT
    }

    public enum BookingStatus {
        DRAFT, REQUESTED, APPROVED, CONFIRMED, COMPLETED, REJECTED, EXPIRED, CANCELLED
    }

    public enum PaymentStatus {
        NOT_REQUIRED, PENDING, INITIATED, SUCCEEDED, FAILED, REFUNDED
    }

    public enum BookingDecisionAction {
        APPROVE, CONFIRM, REJECT
    }

    public record ParticipationRequest(
            long id,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long industryId,
            String industryName,
            Long sessionId,
            String sessionTitle,
            String sessionStartAt,
            String sessionEndAt,
            long studentUserId,
            String studentName,
            String studentEmail,
            long collegeId,
            String collegeName,
            String departmentName,
            String rollNumber,
            String reason,
            String learningObjectives,
            String additionalNotes,
            boolean eligibilityConfirmed,
            boolean safetyAcknowledged,
            ParticipationStatus status,
            String reviewerRemarks,
            String reviewedByName,
            String reviewedAt,
            String createdAt,
            String updatedAt) {}

    public record ParticipationRequestPage(
            List<ParticipationRequest> items,
            long total,
            int page,
            int size) {}

    public record BookingParticipant(
            long userId,
            String name,
            String email,
            String rollNumber,
            String departmentName,
            Long nominationId) {}

    public record BookingHistoryEntry(
            long id,
            long actorId,
            String actorName,
            String fromStatus,
            String toStatus,
            String reason,
            String occurredAt) {}

    public record Booking(
            long id,
            String bookingReference,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long industryId,
            String industryName,
            long collegeId,
            String collegeName,
            long sessionId,
            String sessionTitle,
            String sessionStartAt,
            String sessionEndAt,
            int sessionCapacity,
            int sessionBookedCount,
            String location,
            Long departmentId,
            String departmentName,
            int participantCount,
            List<BookingParticipant> participants,
            PricingType pricingType,
            BigDecimal perParticipantFee,
            BigDecimal totalAmount,
            String currency,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            String eligibilityCriteria,
            String safetyNotes,
            String additionalRequirements,
            Long approvedParticipationRequestId,
            String decisionReason,
            String decisionAt,
            List<BookingHistoryEntry> statusHistory,
            String createdAt,
            String updatedAt) {}

    public record BookingPage(List<Booking> items, long total, int page, int size) {}

    public record ParticipationSubmit(
            long opportunityId,
            Long sessionId,
            String reason,
            String learningObjectives,
            String additionalNotes,
            boolean eligibilityConfirmed,
            boolean safetyAcknowledged) {}

    public record ParticipationFilters(
            String search,
            String exposureType,
            String status,
            int page,
            int size) {}

    public record CollegeBookingCreate(
            long opportunityId,
            long sessionId,
            Long departmentId,
            String departmentName,
            int participantCount,
            List<Long> selectedStudentIds,
            String additionalRequirements,
            Long approvedParticipationRequestId,
            Boolean submitImmediately) {}

    public record BookingFilters(
            String search,
            String exposureType,
            String bookingStatus,
            String paymentStatus,
            int page,
            int size) {}
}
