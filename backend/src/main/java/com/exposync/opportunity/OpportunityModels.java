package com.exposync.opportunity;

import java.math.BigDecimal;
import java.util.List;

public final class OpportunityModels {
    private OpportunityModels() {}

    public enum ExposureType {
        INDUSTRIAL_VISIT,
        PRACTICAL_TRAINING,
        PROFESSIONAL_SHADOWING,
        LIVE_INDUSTRY_PROJECT,
        SUPERVISED_EQUIPMENT_USAGE
    }

    public enum OpportunityStatus {
        DRAFT, PUBLISHED, PAUSED, ARCHIVED
    }

    public enum DeliveryMode {
        ON_SITE, HYBRID, REMOTE
    }

    public enum PricingType {
        FREE, PAID
    }

    public enum SessionState {
        SCHEDULED, OPEN, FULL, CANCELLED, COMPLETED
    }

    public record Opportunity(
            long id,
            long industryId,
            String industryName,
            String title,
            ExposureType exposureType,
            String description,
            DeliveryMode deliveryMode,
            String location,
            PricingType pricingType,
            BigDecimal basePrice,
            String currency,
            String eligibilityCriteria,
            String safetyNotes,
            OpportunityStatus status,
            long sessionCount,
            long availableSessionsCount,
            String nextSessionStartAt,
            String updatedAt) {}

    public record OpportunitySession(
            long id,
            long opportunityId,
            String title,
            String startAt,
            String endAt,
            int capacity,
            int bookedCount,
            PricingType pricingType,
            BigDecimal price,
            String currency,
            SessionState state) {}

    public record OpportunityPage(List<Opportunity> items, long total, int page, int size) {}

    public record OpportunityDetails(Opportunity opportunity, List<OpportunitySession> sessions) {}

    public record OpportunitySave(
            String title,
            ExposureType exposureType,
            String description,
            DeliveryMode deliveryMode,
            String location,
            PricingType pricingType,
            BigDecimal basePrice,
            String currency,
            String eligibilityCriteria,
            String safetyNotes,
            OpportunityStatus status) {}

    public record SessionSave(
            String title,
            String startAt,
            String endAt,
            int capacity,
            PricingType pricingType,
            BigDecimal price,
            String currency,
            SessionState state) {}

    public record IndustryFilters(
            String search,
            String exposureType,
            String status,
            String pricingType,
            int page,
            int size) {}

    public record DiscoveryFilters(
            String search,
            String exposureType,
            String location,
            String deliveryMode,
            String pricingType,
            String startDate,
            String endDate,
            String availability,
            int page,
            int size) {}
}
