package com.exposync.payment;

import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.opportunity.OpportunityModels.PricingType;

import java.math.BigDecimal;
import java.util.List;

public final class PaymentModels {
    private PaymentModels() {}

    public record PaymentAttemptEntry(
            long id,
            int attemptNumber,
            String eventType,
            PaymentStatus status,
            String providerOrderId,
            String providerPaymentId,
            String details,
            String occurredAt) {}

    public record PaymentRecord(
            long id,
            String paymentReference,
            long bookingId,
            String bookingReference,
            String opportunityTitle,
            long industryId,
            String industryName,
            long collegeId,
            String collegeName,
            int participantCount,
            BigDecimal perParticipantFee,
            BigDecimal totalAmount,
            long amountMinor,
            String currency,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            String provider,
            String providerKeyId,
            String providerOrderId,
            String providerPaymentId,
            String transactionReference,
            int attemptNumber,
            String acknowledgementNote,
            String failureReason,
            boolean reconciliationRequired,
            String reconciliationReason,
            boolean testMode,
            String initiatedByName,
            String verifiedAt,
            String settledAt,
            String createdAt,
            String updatedAt,
            List<PaymentAttemptEntry> attempts) {}

    public record PaymentPage(
            List<PaymentRecord> items,
            long total,
            int page,
            int size) {}

    public record BookingPaymentSummary(
            long bookingId,
            String bookingReference,
            String opportunityTitle,
            PricingType pricingType,
            int participantCount,
            BigDecimal perParticipantFee,
            BigDecimal totalAmount,
            long amountMinor,
            String currency,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            boolean paymentAllowed,
            boolean providerConfigured,
            PaymentRecord latestTransaction) {}

    public record PaymentFilters(
            String search,
            String status,
            int page,
            int size) {}

    public record PaymentVerifyInput(
            String providerOrderId,
            String providerPaymentId,
            String providerSignature) {}

    public record WebhookProcessResult(
            String eventId,
            String eventType,
            String processingStatus,
            Long paymentId,
            Long bookingId,
            PaymentStatus paymentStatus,
            BookingStatus bookingStatus,
            boolean reconciliationRequired) {}
}
