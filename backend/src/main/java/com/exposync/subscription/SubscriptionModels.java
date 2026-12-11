package com.exposync.subscription;

import com.exposync.booking.BookingModels.PaymentStatus;

import java.math.BigDecimal;
import java.util.List;

public final class SubscriptionModels {
    private SubscriptionModels() {}

    public enum SubscriptionStatus {
        ACTIVE,
        TRIAL,
        PENDING_PAYMENT,
        EXPIRED,
        CANCELLED
    }

    public enum PlanAudience {
        COLLEGE,
        INDUSTRY,
        BOTH
    }

    public enum OrganizationKind {
        COLLEGE,
        INDUSTRY
    }

    public enum BillingInterval {
        FREE_TIER,
        MONTHLY,
        YEARLY,
        ONGOING
    }

    public enum SubscriptionChangeAction {
        ACTIVATE,
        RENEW,
        UPGRADE
    }

    public enum AdminSubscriptionAction {
        ACTIVATE,
        SUSPEND,
        EXPIRE
    }

    public record SubscriptionPlanRecord(
            long id,
            String code,
            String name,
            String description,
            PlanAudience audience,
            BigDecimal priceAmount,
            String currency,
            BillingInterval billingInterval,
            Integer durationMonths,
            boolean freeTier,
            int trialDays,
            boolean active,
            List<String> features,
            Integer maxOpportunities,
            Integer maxBookingsPerMonth,
            Integer maxStaffSeats,
            String createdAt,
            String updatedAt) {}

    public record OrganizationSubscriptionRecord(
            long id,
            String subscriptionReference,
            long organizationId,
            String organizationName,
            OrganizationKind organizationKind,
            long planId,
            String planCode,
            String planName,
            SubscriptionStatus status,
            String startsAt,
            String expiresAt,
            String cancelledAt,
            boolean freeTier,
            BigDecimal priceAmount,
            String currency,
            BillingInterval billingInterval,
            Integer usedOpportunities,
            Integer maxOpportunities,
            Integer usedBookingsThisMonth,
            Integer maxBookingsPerMonth,
            Integer usedStaffSeats,
            Integer maxStaffSeats,
            String latestPaymentReference,
            String latestPaymentStatus,
            String createdAt) {}

    public record SubscriptionHistoryItemRecord(
            long id,
            String subscriptionReference,
            String planName,
            SubscriptionStatus status,
            String startsAt,
            String endsAt,
            BigDecimal amountPaid,
            String currency,
            String paymentReference,
            String recordedAt) {}

    public record SubscriptionEntitlementSummary(
            long organizationId,
            String organizationName,
            OrganizationKind organizationKind,
            SubscriptionStatus subscriptionStatus,
            String planCode,
            String planName,
            boolean freeInitialAccess,
            boolean effectiveAccess,
            List<String> features,
            Integer usedOpportunities,
            Integer maxOpportunities,
            Integer usedBookingsThisMonth,
            Integer maxBookingsPerMonth,
            Integer usedStaffSeats,
            Integer maxStaffSeats,
            String startsAt,
            String expiresAt,
            String enforcementPolicy) {}

    public record OrganizationSubscriptionOverview(
            OrganizationSubscriptionRecord current,
            OrganizationSubscriptionRecord pendingCheckout,
            List<SubscriptionHistoryItemRecord> history,
            SubscriptionEntitlementSummary entitlements) {}

    public record SubscriptionStatusHistoryEntry(
            long id,
            long subscriptionId,
            String eventType,
            String previousStatus,
            SubscriptionStatus newStatus,
            Long actorUserId,
            String actorName,
            String reason,
            String occurredAt) {}

    public record SubscriptionPaymentAttemptEntry(
            long id,
            int attemptNumber,
            String eventType,
            PaymentStatus status,
            String providerOrderId,
            String providerPaymentId,
            String details,
            String occurredAt) {}

    public record SubscriptionTransactionRecord(
            long id,
            String paymentReference,
            long subscriptionId,
            String subscriptionReference,
            long organizationId,
            String organizationName,
            OrganizationKind organizationKind,
            String planName,
            BigDecimal amount,
            long amountMinor,
            String currency,
            SubscriptionStatus subscriptionStatus,
            PaymentStatus paymentStatus,
            String provider,
            String providerKeyId,
            String providerOrderId,
            String providerPaymentId,
            int attemptNumber,
            String failureReason,
            boolean reconciliationRequired,
            String reconciliationReason,
            boolean testMode,
            String initiatedByName,
            String verifiedAt,
            String settledAt,
            String createdAt,
            String updatedAt,
            List<SubscriptionPaymentAttemptEntry> attempts) {}

    public record SubscriptionAdminDetail(
            OrganizationSubscriptionRecord subscription,
            List<SubscriptionStatusHistoryEntry> history,
            List<SubscriptionTransactionRecord> transactions) {}

    public record SubscriptionAdminSummary(
            long totalSubscriptions,
            long totalActive,
            long totalTrial,
            long totalPendingPayment,
            long totalExpired,
            long totalCancelled,
            long collegeSubscriptions,
            long industrySubscriptions,
            long freeTierActiveCount,
            long paidTierActiveCount) {}

    public record SubscriptionPage<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages) {}

    public record CreatePlanInput(
            String code,
            String name,
            String description,
            PlanAudience audience,
            BigDecimal priceAmount,
            String currency,
            BillingInterval billingInterval,
            Integer durationMonths,
            boolean freeTier,
            Integer trialDays,
            Integer maxOpportunities,
            Integer maxBookingsPerMonth,
            Integer maxStaffSeats,
            List<String> features) {}

    public record UpdatePlanInput(
            String name,
            String description,
            PlanAudience audience,
            BigDecimal priceAmount,
            String currency,
            BillingInterval billingInterval,
            Integer durationMonths,
            boolean freeTier,
            Integer trialDays,
            Integer maxOpportunities,
            Integer maxBookingsPerMonth,
            Integer maxStaffSeats,
            List<String> features) {}

    public record AdminSubscriptionFilters(
            String search,
            String organizationKind,
            String status,
            String planCode,
            int page,
            int size) {}

    public record SubscriptionPaymentVerifyInput(
            String providerOrderId,
            String providerPaymentId,
            String providerSignature) {}
}
